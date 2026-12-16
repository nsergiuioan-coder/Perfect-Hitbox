package perfecthitbox.client.mixin;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import perfecthitbox.client.Preload;

@Pseudo
@Mixin(targets="software.bernie.geckolib.cache.object.GeoCube", remap=false)
abstract class GeoCubeMixin implements Preload.Baked {
    @Unique private Preload.Shape perfecthitbox$shape;
    @Override public Preload.Shape perfecthitbox$getShape() { return perfecthitbox$shape; }

    @Inject(method="<init>", at=@At("RETURN"), require=0)
    private void perfecthitbox$bake(CallbackInfo ci) {
        if (Preload.enabled()) perfecthitbox$shape = Preload.geo(this);
    }
}
