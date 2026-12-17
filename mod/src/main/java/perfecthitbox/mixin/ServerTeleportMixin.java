package perfecthitbox.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import perfecthitbox.Melee;

@Mixin(Entity.class)
abstract class ServerTeleportMixin {
    // Both same-level Entity.teleportTo overloads call this, even without
    // passengers. Cross-level teleports create a new entity with no trail.
    @Inject(method="teleportPassengers",at=@At("HEAD"))
    private void perfecthitbox$clearTeleportHistory(CallbackInfo info) {
        Entity entity=(Entity)(Object)this;
        if(!(entity.level() instanceof ServerLevel))return;
        if(entity instanceof Mob mob)Melee.resetTrail(mob);
        if(entity.isVehicle()){
            for(Entity passenger:entity.getIndirectPassengers())
                if(passenger instanceof Mob rider)Melee.resetTrail(rider);
        }
    }
}
