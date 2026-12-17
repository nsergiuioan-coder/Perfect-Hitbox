package perfecthitbox.mixin;

import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.ClassTreeIdRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SynchedEntityData.class)
public interface SyncedFields {
    @Accessor("itemsById") SynchedEntityData.DataItem<?>[] perfecthitbox$items();
    @Accessor("ID_REGISTRY") static ClassTreeIdRegistry perfecthitbox$registry(){
        throw new AssertionError();
    }
}
