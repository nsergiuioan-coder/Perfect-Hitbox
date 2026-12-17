package perfecthitbox.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import perfecthitbox.client.AlignedBuffer;

@Mixin(HierarchicalModel.class)
abstract class HierarchyMixin {
    @ModifyExpressionValue(method="renderToBuffer",require=0,at=@At(value="INVOKE",target=
        "Lnet/minecraft/client/model/HierarchicalModel;root()Lnet/minecraft/client/model/geom/ModelPart;"))
    private ModelPart perfecthitbox$body(ModelPart root,@Local(argsOnly=true) VertexConsumer sink){
        if(sink instanceof AlignedBuffer.Deferred deferred)deferred.body(root);
        return root;
    }
}
