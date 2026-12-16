package perfecthitbox.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import perfecthitbox.client.Capture;
import perfecthitbox.client.ShadowPick;

@Mixin(EntityRenderDispatcher.class)
abstract class EntityRenderMixin {
    @Inject(method = "onResourceManagerReload", at = @At("HEAD"))
    private void perfecthitbox$invalidate(CallbackInfo info) { ShadowPick.reload(); }

    @WrapOperation(method = "render", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/renderer/entity/EntityRenderer;render(Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private void perfecthitbox$render(EntityRenderer<?> renderer, Entity entity, float yaw,
            float partial, PoseStack stack, MultiBufferSource buffers, int light, Operation<Void> render) {
        Capture capture = Capture.begin(entity.getUUID(), Capture.frame());
        capture.attach(buffers, stack);
        render.call(renderer, entity, yaw, partial, stack, capture, light);
        capture.publish(partial);
    }
}
