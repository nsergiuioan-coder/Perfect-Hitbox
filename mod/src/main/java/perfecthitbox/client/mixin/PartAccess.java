package perfecthitbox.client.mixin;

import java.util.List;
import java.util.Map;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ModelPart.class)
public interface PartAccess {
    @Accessor("cubes") List<ModelPart.Cube> perfecthitbox$cubes();
    @Accessor("children") Map<String,ModelPart> perfecthitbox$children();
}
