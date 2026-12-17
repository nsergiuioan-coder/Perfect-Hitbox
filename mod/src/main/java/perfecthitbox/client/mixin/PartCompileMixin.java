package perfecthitbox.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import perfecthitbox.client.AlignedBuffer;

/** A single compile call for a preflighted part. Child renders continue to
 * receive the scoped pass and the original pose stack. */
@Mixin(ModelPart.class)
abstract class PartCompileMixin {
    private static final String PH_RENDER_PART="render(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V";

    @WrapWithCondition(method=PH_RENDER_PART,require=0,at=@At(value="INVOKE",target=
        "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V"))
    private boolean perfecthitbox$push(PoseStack stack,@Local(argsOnly=true) VertexConsumer sink){
        return !(sink instanceof AlignedBuffer.Deferred deferred && deferred.pushed((ModelPart)(Object)this,stack));
    }

    @WrapWithCondition(method=PH_RENDER_PART,require=0,at=@At(value="INVOKE",target=
        "Lnet/minecraft/client/model/geom/ModelPart;translateAndRotate(Lcom/mojang/blaze3d/vertex/PoseStack;)V"))
    private boolean perfecthitbox$place(ModelPart part,PoseStack stack,@Local(argsOnly=true) VertexConsumer sink){
        return !(sink instanceof AlignedBuffer.Deferred deferred && deferred.placed(part,stack));
    }

    @ModifyExpressionValue(method=PH_RENDER_PART,require=0,at=@At(value="INVOKE",target=
        "Lcom/mojang/blaze3d/vertex/PoseStack;last()Lcom/mojang/blaze3d/vertex/PoseStack$Pose;"))
    private PoseStack.Pose perfecthitbox$pose(PoseStack.Pose pose,@Local(argsOnly=true) VertexConsumer sink){
        return sink instanceof AlignedBuffer.Deferred deferred?
            deferred.part((ModelPart)(Object)this,pose):pose;
    }

    @ModifyArg(method=PH_RENDER_PART,require=0,index=1,at=@At(value="INVOKE",target=
        "Lnet/minecraft/client/model/geom/ModelPart;compile(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V"))
    private VertexConsumer perfecthitbox$stream(VertexConsumer sink){
        return sink instanceof AlignedBuffer.Deferred deferred?deferred.stream():sink;
    }
}
