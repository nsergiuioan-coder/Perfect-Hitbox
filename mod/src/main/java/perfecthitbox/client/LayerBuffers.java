package perfecthitbox.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;

/** Unknown render layers can draw a body and then delegate a held item to
 * vanilla. Keep the body while sending the item to the original visual path.
 * The isolated CPU pass has no visual destination. */
public final class LayerBuffers implements MultiBufferSource {
    private final MultiBufferSource geometry, visible;

    LayerBuffers(MultiBufferSource geometry, MultiBufferSource visible) {
        this.geometry = geometry;
        this.visible = visible;
    }

    @Override public VertexConsumer getBuffer(RenderType type) {
        return geometry.getBuffer(type);
    }

    public MultiBufferSource heldItem() {
        return visible == null ? ClickGeometry.discard() : visible;
    }
}
