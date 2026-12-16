package perfecthitbox.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import perfecthitbox.Melee;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class ServerAttackMixin {
    @WrapOperation(method="handleInteract",at=@At(value="INVOKE",target=
        "Lnet/minecraft/server/level/ServerPlayer;canInteractWithEntity(Lnet/minecraft/world/phys/AABB;D)Z"))
    private boolean perfecthitbox$validate(ServerPlayer player,AABB box,double margin,
            Operation<Boolean> original,ServerboundInteractPacket packet) {
        var target=packet.getTarget(player.serverLevel());
        if(Melee.root(target)==null)return original.call(player,box,margin);
        var action=new perfecthitbox.AttackAction();
        packet.dispatch(action);
        if(!action.attack)return original.call(player,box,margin);
        return Melee.allow(player,target);
    }
}
