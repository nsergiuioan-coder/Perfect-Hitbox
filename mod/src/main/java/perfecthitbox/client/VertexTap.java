package perfecthitbox.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import perfecthitbox.Assembler;

/** Forward first. Preserve the fast packed overload as well as chained writes. */
record VertexTap(VertexConsumer delegate, Capture owner, Assembler stream) implements VertexConsumer {
    @Override public VertexConsumer addVertex(float x, float y, float z) {
        delegate.addVertex(x, y, z);
        owner.accept(stream, x, y, z);
        return this;
    }

    @Override public void addVertex(float x, float y, float z, int color, float u, float v,
                                    int overlay, int light, float nx, float ny, float nz) {
        delegate.addVertex(x, y, z, color, u, v, overlay, light, nx, ny, nz);
        owner.accept(stream, x, y, z);
    }

    @Override public VertexConsumer setColor(int r, int g, int b, int a) {
        delegate.setColor(r, g, b, a);
        return this;
    }
    @Override public VertexConsumer setColor(int argb) { delegate.setColor(argb); return this; }
    @Override public VertexConsumer setUv(float u, float v) { delegate.setUv(u, v); return this; }
    @Override public VertexConsumer setUv1(int u, int v) { delegate.setUv1(u, v); return this; }
    @Override public VertexConsumer setUv2(int u, int v) { delegate.setUv2(u, v); return this; }
    @Override public VertexConsumer setLight(int light) { delegate.setLight(light); return this; }
    @Override public VertexConsumer setOverlay(int overlay) { delegate.setOverlay(overlay); return this; }
    @Override public VertexConsumer setNormal(float x, float y, float z) {
        delegate.setNormal(x, y, z);
        return this;
    }
    @Override public VertexConsumer misc(VertexFormatElement element, int... data) {
        delegate.misc(element, data);
        return this;
    }
}
