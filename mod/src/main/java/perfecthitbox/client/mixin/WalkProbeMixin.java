package perfecthitbox.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import perfecthitbox.client.TransitionCapture;

/** Change only the two renderer inputs during an operator's extra sample. */
@Mixin(LivingEntityRenderer.class)
abstract class WalkProbeMixin {
    @ModifyExpressionValue(method="render",at=@At(value="INVOKE",target=
        "Lnet/minecraft/world/entity/WalkAnimationState;speed(F)F"))
    private float perfecthitbox$walkSpeed(float value,@Local(argsOnly=true) LivingEntity actor){
        return TransitionCapture.speed(actor,value);
    }

    @ModifyExpressionValue(method="render",at=@At(value="INVOKE",target=
        "Lnet/minecraft/world/entity/WalkAnimationState;position(F)F"))
    private float perfecthitbox$walkPosition(float value,@Local(argsOnly=true) LivingEntity actor){
        return TransitionCapture.phase(actor,value);
    }
}
