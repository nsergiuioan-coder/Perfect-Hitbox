package perfecthitbox.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.layers.SheepFurLayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import perfecthitbox.client.Capture;

@Mixin(LivingEntityRenderer.class)
abstract class LivingLayerMixin {
    @WrapOperation(method = "render", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/renderer/entity/layers/RenderLayer;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/Entity;FFFFFF)V"))
    private void perfecthitbox$layer(RenderLayer<?, ?> layer, PoseStack stack, MultiBufferSource buffers,
            int light, Entity entity, float swing, float speed, float partial, float age, float yaw,
            float pitch, Operation<Void> render) {
        if (buffers instanceof Capture capture && !(layer instanceof SheepFurLayer))
            buffers = capture.decoration();
        render.call(layer, stack, buffers, light, entity, swing, speed, partial, age, yaw, pitch);
    }
}
