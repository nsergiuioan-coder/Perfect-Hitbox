package perfecthitbox.client;

import com.mojang.blaze3d.vertex.PoseStack;
public interface StackAccess {
    int perfecthitbox$depth(PoseStack.Pose parent);
    boolean perfecthitbox$contains(PoseStack.Pose entry);
    boolean perfecthitbox$push(PoseStack.Pose expected,PoseStack.Pose entry);
}
