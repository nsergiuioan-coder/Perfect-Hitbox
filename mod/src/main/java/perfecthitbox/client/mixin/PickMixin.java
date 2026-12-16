package perfecthitbox.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import perfecthitbox.client.ShadowPick;

@Mixin(GameRenderer.class)
abstract class PickMixin {
    // Observe the actual terrain trace even when the final native result is an entity.
    @WrapOperation(method = "pick(Lnet/minecraft/world/entity/Entity;DDF)Lnet/minecraft/world/phys/HitResult;",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;pick(DFZ)Lnet/minecraft/world/phys/HitResult;"))
    private HitResult perfecthitbox$trace(Entity camera, double range, float partial, boolean fluids,
            Operation<HitResult> trace, Entity entity, double blockReach, double entityReach, float dt) {
        HitResult result = trace.call(camera, range, partial, fluids);
        ShadowPick.trace(camera, partial, entityReach, result);
        return result;
    }
}
