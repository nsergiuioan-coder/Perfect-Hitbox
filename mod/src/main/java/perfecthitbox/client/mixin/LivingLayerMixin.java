package perfecthitbox.client.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import net.minecraft.world.entity.LivingEntity;
import perfecthitbox.client.Capture;
import perfecthitbox.client.ClickGeometry;

@Mixin(LivingEntityRenderer.class)
abstract class LivingLayerMixin {
    // The first boolean local is shouldSit. Ask the renderer to apply its
    // normal riding animation to the detached probe only. No mount, passenger
    // list or game event is created. The live renderer always keeps its value.
    @ModifyVariable(method="render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at=@At(value="STORE",ordinal=0),ordinal=0)
    private boolean perfecthitbox$seat(boolean original,LivingEntity subject){
        return original || ClickGeometry.recordingSeat(subject);
    }

    // Keep the original typed call. Only the buffer varies during sampling.
    @ModifyArg(method = "render", index=1, at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/renderer/entity/layers/RenderLayer;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/Entity;FFFFFF)V"))
    private MultiBufferSource perfecthitbox$layer(MultiBufferSource buffers,@Local RenderLayer<?, ?> layer) {
        if (buffers instanceof perfecthitbox.client.AlignedBuffer aligned) return aligned.layer(layer);
        if (buffers instanceof Capture capture) return capture.layer(layer);
        if (buffers instanceof perfecthitbox.client.DebugMesh debug) return debug.layer(layer);
        if (buffers instanceof ClickGeometry click) return click.layer(layer);
        return buffers;
    }
}
