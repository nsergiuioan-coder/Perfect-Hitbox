package perfecthitbox.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import perfecthitbox.Melee;

@Mixin(ServerEntity.class)
abstract class MovementMixin {
    @Shadow @Final private Entity entity;

    @ModifyExpressionValue(method="sendChanges",require=0,at=@At(value="FIELD",
        target="Lnet/minecraft/server/level/ServerEntity;updateInterval:I"))
    private int perfecthitbox$catchUp(int interval){
        return entity instanceof Mob mob && Melee.catchUp(mob,(ServerEntity)(Object)this,interval)?1:interval;
    }

    @Inject(method="sendChanges",at=@At("RETURN"))
    private void perfecthitbox$trackMotion(CallbackInfo info) {
        if(entity instanceof Mob mob)Melee.sent(mob,(ServerEntity)(Object)this);
    }
}
