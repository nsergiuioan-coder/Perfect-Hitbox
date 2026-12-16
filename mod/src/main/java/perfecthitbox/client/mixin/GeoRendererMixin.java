package perfecthitbox.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import perfecthitbox.client.Preload;

@Pseudo
@Mixin(targets="software.bernie.geckolib.renderer.GeoRenderer", remap=false)
interface GeoRendererMixin {
    @Inject(method="renderCube(Lcom/mojang/blaze3d/vertex/PoseStack;Lsoftware/bernie/geckolib/cache/object/GeoCube;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V", require=0, at=@At(value="INVOKE",
        target="Lsoftware/bernie/geckolib/cache/object/GeoCube;quads()[Lsoftware/bernie/geckolib/cache/object/GeoQuad;"))
    private void perfecthitbox$begin(PoseStack stack, @Coerce Object cube, VertexConsumer sink,
                                     int light, int overlay, int color, CallbackInfo ci) {
        if ((perfecthitbox.client.ClickGeometry.sampling() || perfecthitbox.client.Capture.tracking())
                && Preload.enabled() && cube instanceof Preload.Baked baked && Preload.stockQuads(this))
            Preload.begin(sink, baked.perfecthitbox$getShape(), stack.last().pose());
    }

    @Inject(method="renderCube(Lcom/mojang/blaze3d/vertex/PoseStack;Lsoftware/bernie/geckolib/cache/object/GeoCube;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V", require=0, at=@At("RETURN"))
    private void perfecthitbox$end(PoseStack stack, @Coerce Object cube, VertexConsumer sink,
                                   int light, int overlay, int color, CallbackInfo ci) {
        if(perfecthitbox.client.ClickGeometry.sampling() || perfecthitbox.client.Capture.tracking())Preload.end(sink);
    }
}
