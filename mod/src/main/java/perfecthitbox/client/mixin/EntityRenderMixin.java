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
import perfecthitbox.client.ClickGeometry;
import perfecthitbox.client.DebugMesh;
import perfecthitbox.client.ShadowPick;

@Mixin(EntityRenderDispatcher.class)
abstract class EntityRenderMixin {
    @Inject(method = "onResourceManagerReload", at = @At("HEAD"))
    private void perfecthitbox$invalidate(CallbackInfo info) { ShadowPick.reload(); }

    @WrapOperation(method = "render", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/renderer/entity/EntityRenderer;render(Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private void perfecthitbox$render(EntityRenderer<?> renderer, Entity entity, float yaw,
            float partial, PoseStack stack, MultiBufferSource buffers, int light, Operation<Void> render) {
        if (ClickGeometry.sampling()) {
            render.call(renderer,entity,yaw,partial,stack,ClickGeometry.discard(),light);
            return;
        }
        var debug=DebugMesh.open(entity,buffers,stack.last().pose());
        if(debug!=null) {
            render.call(renderer,entity,yaw,partial,stack,debug,light);
            debug.finish(entity);
            return;
        }
        if(!Capture.tracking()) {
            render.call(renderer,entity,yaw,partial,stack,buffers,light);
            return;
        }
        Capture capture = Capture.begin(entity.getUUID(), Capture.frame());
        capture.attach(buffers, stack);
        var pose = capture.prepare(renderer,entity,partial,stack.last().pose());
        render.call(renderer, entity, yaw, partial, stack, pose==null ? capture : buffers, light);
        if (pose==null) capture.publish(partial);
        else capture.publishPrepared(partial,pose);
    }

    @Inject(method="renderHitbox",at=@At("HEAD"),cancellable=true)
    private static void perfecthitbox$sections(PoseStack stack,com.mojang.blaze3d.vertex.VertexConsumer lines,
            Entity entity,float partial,float red,float green,float blue,CallbackInfo info){
        if(DebugMesh.draw(entity,lines))info.cancel();
    }
}
