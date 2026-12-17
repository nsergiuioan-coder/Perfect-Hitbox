package perfecthitbox.client.mixin;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import perfecthitbox.client.ClickGeometry;

/** Some renderers fetch the main buffer directly. Keep those writes inside
 * the isolated CPU sampling pass and out of the visible frame. */
@Mixin(MultiBufferSource.BufferSource.class)
abstract class SamplingBufferMixin {
    @Inject(method="getBuffer",at=@At("HEAD"),cancellable=true)
    private void perfecthitbox$capture(RenderType type,CallbackInfoReturnable<VertexConsumer> cir){
        var capture=ClickGeometry.captureFor(this);
        if(capture!=null)cir.setReturnValue(capture.getBuffer(type));
    }
}
