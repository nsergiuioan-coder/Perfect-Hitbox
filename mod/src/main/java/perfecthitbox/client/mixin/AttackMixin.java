package perfecthitbox.client.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import perfecthitbox.client.AttackPick;

@Mixin(Minecraft.class)
abstract class AttackMixin {
    // NeoForge has accepted the initial left click. Do not intercept held mining,
    // modify the vanilla target or initiate another attack.
    @Inject(method="startAttack", at=@At(value="INVOKE",
        target="Lnet/minecraft/world/phys/HitResult;getType()Lnet/minecraft/world/phys/HitResult$Type;",ordinal=0))
    private void perfecthitbox$click(CallbackInfoReturnable<Boolean> callback) {
        AttackPick.capture();
    }
}
