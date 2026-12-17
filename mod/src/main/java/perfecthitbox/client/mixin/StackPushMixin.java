package perfecthitbox.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayDeque;
import java.util.Deque;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import perfecthitbox.client.StackAccess;

@Mixin(PoseStack.class)
abstract class StackPushMixin implements StackAccess {
    @Shadow @Final private Deque<PoseStack.Pose> poseStack;
    @Unique private PoseStack.Pose perfecthitbox$parent,perfecthitbox$entry;

    @Override public int perfecthitbox$depth(PoseStack.Pose parent){
        return perfecthitbox$parent==null && poseStack.getClass()==ArrayDeque.class &&
            poseStack.peekLast()==parent?poseStack.size():-1;
    }
    @Override public boolean perfecthitbox$contains(PoseStack.Pose entry){
        return poseStack.contains(entry);
    }
    @Override public boolean perfecthitbox$push(PoseStack.Pose expected,PoseStack.Pose entry){
        perfecthitbox$parent=expected;
        perfecthitbox$entry=entry;
        try{
            ((PoseStack)(Object)this).pushPose();
            return poseStack.peekLast()==entry;
        }finally{
            perfecthitbox$entry=perfecthitbox$parent=null;
        }
    }

    // Leave pushPose, popPose and stack management entirely to the renderer.
    // Replace only the copy allocation on a scoped, preflighted leaf draw.
    @WrapOperation(method="pushPose",require=0,at=@At(value="NEW",target=
        "(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;)Lcom/mojang/blaze3d/vertex/PoseStack$Pose;"))
    private PoseStack.Pose perfecthitbox$copy(PoseStack.Pose parent,Operation<PoseStack.Pose> original){
        var entry=perfecthitbox$entry;
        if(entry==null || parent!=perfecthitbox$parent || parent==entry ||
             ((NormalAccess)(Object)parent).perfecthitbox$trusted()!=((NormalAccess)(Object)entry).perfecthitbox$trusted())
            return original.call(parent);
        // Consume just the candidate. Keep the parent occupied until pushPose
        // returns, including between this constructor and Deque.addLast.
        perfecthitbox$entry=null;
        entry.pose().set(parent.pose());
        entry.normal().set(parent.normal());
        return entry;
    }
}
