package perfecthitbox.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import perfecthitbox.client.AttackPick;

@Mixin(Minecraft.class)
abstract class AttackMixin {
    // Change only the two local reads after NeoForge accepts the click.
    // The global crosshair, block interaction and hand swing remain vanilla.
    @ModifyExpressionValue(method="startAttack",at=@At(value="FIELD",ordinal=1,
        target="Lnet/minecraft/client/Minecraft;hitResult:Lnet/minecraft/world/phys/HitResult;"))
    private HitResult perfecthitbox$select(HitResult original,@Share("choice") LocalRef<HitResult> choice) {
        HitResult result=AttackPick.select(original);
        choice.set(result);
        return result;
    }

    @ModifyExpressionValue(method="startAttack",at=@At(value="FIELD",ordinal=2,
        target="Lnet/minecraft/client/Minecraft;hitResult:Lnet/minecraft/world/phys/HitResult;"))
    private HitResult perfecthitbox$target(HitResult original,@Share("choice") LocalRef<HitResult> choice) {
        return choice.get()==null?original:choice.get();
    }
}
