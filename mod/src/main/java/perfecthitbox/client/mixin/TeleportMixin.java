package perfecthitbox.client.mixin;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import perfecthitbox.client.ShadowPick;

@Mixin(ClientPacketListener.class)
abstract class TeleportMixin {
    // At RETURN the packet has run on the client thread, including lerped teleports.
    @Inject(method = "handleTeleportEntity", at = @At("RETURN"))
    private void perfecthitbox$teleport(ClientboundTeleportEntityPacket packet, CallbackInfo info) {
        ShadowPick.teleport(packet.getId());
    }
}
