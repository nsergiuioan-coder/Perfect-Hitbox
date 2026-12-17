package perfecthitbox.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import perfecthitbox.client.Capture;
import perfecthitbox.client.ClickGeometry;

@Mixin(LivingEntityRenderer.class)
abstract class LivingLayerMixin {
    @WrapOperation(method = "render", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/renderer/entity/layers/RenderLayer;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/Entity;FFFFFF)V"))
    private void perfecthitbox$layer(RenderLayer<?, ?> layer, PoseStack stack, MultiBufferSource buffers,
            int light, Entity entity, float swing, float speed, float partial, float age, float yaw,
            float pitch, Operation<Void> render) {
        if (buffers instanceof Capture capture) buffers = capture.layer(layer);
        else if (buffers instanceof perfecthitbox.client.DebugMesh debug) buffers = debug.layer(layer);
        else if (buffers instanceof ClickGeometry click) buffers = click.layer(layer);
        render.call(layer, stack, buffers, light, entity, swing, speed, partial, age, yaw, pitch);
    }
}
