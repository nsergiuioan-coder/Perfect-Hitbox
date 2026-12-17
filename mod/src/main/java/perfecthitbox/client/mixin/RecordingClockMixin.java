package perfecthitbox.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import perfecthitbox.client.ClickGeometry;

@Mixin(Minecraft.class)
abstract class RecordingClockMixin {
    @ModifyReturnValue(method="getTimer",at=@At("RETURN"))
    private DeltaTracker perfecthitbox$recordingClock(DeltaTracker actual){
        return ClickGeometry.recordingPrototype()?DeltaTracker.ONE:actual;
    }
}
