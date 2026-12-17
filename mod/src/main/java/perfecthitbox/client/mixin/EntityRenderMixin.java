package perfecthitbox.client.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import perfecthitbox.client.AlignedBuffer;
import perfecthitbox.client.VisualSession;
import perfecthitbox.client.Capture;
import perfecthitbox.client.ClickGeometry;
import perfecthitbox.client.DebugMesh;
import perfecthitbox.client.ShadowPick;

@Mixin(EntityRenderDispatcher.class)
abstract class EntityRenderMixin {
    @Inject(method = "onResourceManagerReload", at = @At("HEAD"))
    private void perfecthitbox$invalidate(CallbackInfo info) { ShadowPick.reload(); VisualSession.reload(); }

    private static final String PH_RENDER =
        "Lnet/minecraft/client/renderer/entity/EntityRenderer;render(Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";

    @ModifyArg(method="render",index=4,at=@At(value="INVOKE",target=PH_RENDER))
    private MultiBufferSource perfecthitbox$buffer(MultiBufferSource buffers,
            @Local(argsOnly=true) Entity entity,@Local(argsOnly=true,ordinal=1) float partial,
            @Local(argsOnly=true) PoseStack stack,@Local EntityRenderer<?> renderer,
            @Share("after") LocalRef<Runnable> after) {
        if(ClickGeometry.sampling())return ClickGeometry.discard();
        var session=VisualSession.forMob(entity);
        MultiBufferSource target=perfecthitbox$target(buffers,entity,partial,stack,renderer,after,session==null);
        if(session==null)return target;
        var aligned=new AlignedBuffer(target,(net.minecraft.world.entity.Mob)entity,partial,stack.last().pose(),session);
        after.set(aligned.publishing(after.get()));
        return aligned;
    }

    @org.spongepowered.asm.mixin.Unique
    private static MultiBufferSource perfecthitbox$target(MultiBufferSource buffers,Entity entity,float partial,
            PoseStack stack,EntityRenderer<?> renderer,LocalRef<Runnable> after,boolean allowPrepared){
        if(DebugMesh.enabled()){
            var debug=DebugMesh.open(entity,buffers,stack.last().pose());
            if(debug!=null){
                after.set(()->debug.finish(entity));
                return debug;
            }
        }
        if(!Capture.tracking())return buffers;
        Capture capture = Capture.begin(entity.getUUID(), Capture.frame());
        capture.attach(buffers, stack);
        var pose = allowPrepared?capture.prepare(renderer,entity,partial,stack.last().pose()):null;
        after.set(()->{
            if(pose==null)capture.publish(partial);
            else capture.publishPrepared(partial,pose);
        });
        return pose==null ? capture : buffers;
    }

    @Inject(method="render",at=@At(value="INVOKE",target=PH_RENDER,shift=At.Shift.AFTER))
    private void perfecthitbox$after(CallbackInfo info,@Share("after") LocalRef<Runnable> after){
        Runnable finish=after.get();
        if(finish!=null)finish.run();
    }

    // A renderer exception bypasses the normal return hook. Discard the
    // unfinished observation while preserving Minecraft's own crash report.
    @Inject(method="render",require=0,at=@At(value="INVOKE",target=
        "Lnet/minecraft/CrashReport;forThrowable(Ljava/lang/Throwable;Ljava/lang/String;)Lnet/minecraft/CrashReport;"))
    private void perfecthitbox$aborted(CallbackInfo info,@Share("after") LocalRef<Runnable> after){
        if(after.get() instanceof AlignedBuffer aligned)aligned.abort();
    }

    @Inject(method="renderHitbox",at=@At("HEAD"),cancellable=true)
    private static void perfecthitbox$sections(PoseStack stack,com.mojang.blaze3d.vertex.VertexConsumer lines,
            Entity entity,float partial,float red,float green,float blue,CallbackInfo info){
        if(DebugMesh.draw(entity,lines))info.cancel();
    }
}
