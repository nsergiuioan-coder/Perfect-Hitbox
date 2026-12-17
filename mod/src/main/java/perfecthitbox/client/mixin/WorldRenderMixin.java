package perfecthitbox.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import perfecthitbox.client.ShadowPick;
import perfecthitbox.client.Capture;
import perfecthitbox.client.DebugMesh;

@Mixin(LevelRenderer.class)
abstract class WorldRenderMixin {
    @Inject(method = "renderEntity", at = @At("HEAD"))
    private void perfecthitbox$enter(Entity entity, double x, double y, double z, float partial,
            PoseStack stack, MultiBufferSource buffers, CallbackInfo info) {
        if(DebugMesh.enabled() || Capture.tracking())ShadowPick.enter(entity, x, y, z);
    }

    @Inject(method = "renderEntity", at = @At("RETURN"))
    private void perfecthitbox$leave(CallbackInfo info) {
        if(DebugMesh.enabled() || Capture.tracking())ShadowPick.leave();
    }
}
