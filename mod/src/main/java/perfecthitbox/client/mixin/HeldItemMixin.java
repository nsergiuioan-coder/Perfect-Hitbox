package perfecthitbox.client.mixin;

import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import perfecthitbox.client.LayerBuffers;

@Mixin(ItemInHandRenderer.class)
abstract class HeldItemMixin {
    // As with ItemInHandLayer, equipment is not part of the damageable body.
    // Only unwrap our own layer view. Leave normal rendering untouched.
    @ModifyVariable(method="renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at=@At("HEAD"),argsOnly=true,ordinal=0)
    private MultiBufferSource perfecthitbox$heldItem(MultiBufferSource buffers) {
        return buffers instanceof LayerBuffers layer ? layer.heldItem() : buffers;
    }
}
