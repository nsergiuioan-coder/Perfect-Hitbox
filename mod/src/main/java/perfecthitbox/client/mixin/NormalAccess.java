package perfecthitbox.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PoseStack.Pose.class)
public interface NormalAccess {
    @Accessor("trustedNormals") boolean perfecthitbox$trusted();
}
