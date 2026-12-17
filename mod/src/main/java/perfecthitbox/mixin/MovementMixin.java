package perfecthitbox.mixin;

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

    @Inject(method="sendChanges",at=@At("RETURN"))
    private void perfecthitbox$trackMotion(CallbackInfo info) {
        if(entity instanceof Mob mob)Melee.sent(mob,(ServerEntity)(Object)this);
    }
}
