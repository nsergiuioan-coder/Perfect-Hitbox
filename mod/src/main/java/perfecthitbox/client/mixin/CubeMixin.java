package perfecthitbox.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import perfecthitbox.client.Preload;
import perfecthitbox.client.AlignedBuffer;

@Mixin(ModelPart.Cube.class)
abstract class CubeMixin {
    @Unique private Preload.Shape perfecthitbox$shape;

    @Inject(method="<init>", at=@At("RETURN"))
    private void perfecthitbox$bake(CallbackInfo ci) {
        if (!Preload.enabled()) return;
        try {
            // Access from inside Cube, where the private field and its package-private
            // element types are visible. Read the actual ordered, inflated polygons.
            Object[] faces = (Object[]) ModelPart.Cube.class.getDeclaredField("polygons").get(this);
            float[] xyz = new float[faces.length * 12];
            int i = 0;
            for (Object face : faces) {
                Object[] vertices = (Object[]) face.getClass().getField("vertices").get(face);
                if (vertices.length != 4) throw new IllegalArgumentException();
                for (Object vertex : vertices) {
                    var p = (Vector3f) vertex.getClass().getField("pos").get(vertex);
                    xyz[i++] = p.x/16;
                    xyz[i++] = p.y/16;
                    xyz[i++] = p.z/16;
                }
            }
            perfecthitbox$shape = Preload.bake(xyz, false);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Preload.failed();
        }
    }

    @Inject(method="compile", at=@At("HEAD"),cancellable=true)
    private void perfecthitbox$begin(PoseStack.Pose pose, VertexConsumer sink, int light, int overlay, int color, CallbackInfo ci) {
        if(sink instanceof AlignedBuffer.Deferred deferred && perfecthitbox$shape!=null &&
            deferred.defer((ModelPart.Cube)(Object)this,perfecthitbox$shape,pose,light,overlay,color)){
            ci.cancel();
            return;
        }
        if (perfecthitbox$shape != null && (perfecthitbox.client.ClickGeometry.sampling() || perfecthitbox.client.Capture.tracking()))
            Preload.begin(sink, perfecthitbox$shape, pose.pose());
    }

    @Inject(method="compile", at=@At("RETURN"))
    private void perfecthitbox$end(PoseStack.Pose pose, VertexConsumer sink, int light, int overlay, int color, CallbackInfo ci) {
        if (perfecthitbox$shape != null && (perfecthitbox.client.ClickGeometry.sampling() || perfecthitbox.client.Capture.tracking()))
            Preload.end(sink);
    }
}
