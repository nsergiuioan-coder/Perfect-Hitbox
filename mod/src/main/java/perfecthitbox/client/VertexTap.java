package perfecthitbox.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import perfecthitbox.Assembler;

/** Forward first. Preserve the fast packed overload as well as chained writes. */
final class VertexTap implements VertexConsumer {
    private final VertexConsumer delegate;
    private final Capture owner;
    final Assembler.Mode mode;
    final int pass;
    Assembler stream;
    private int remaining = -1;

    VertexTap(VertexConsumer delegate, Capture owner, Assembler.Mode mode, int pass) {
        this.delegate=delegate; this.owner=owner; this.mode=mode; this.pass=pass;
    }
    void begin(Preload.Shape shape, org.joml.Matrix4f matrix, int vertices) {
        if (remaining>=0) owner.invalidate();
        if (owner.offer(shape,matrix,pass,vertices)) remaining=vertices;
    }
    void end() {
        if (remaining>0) owner.invalidate();
        remaining=-1;
    }
    private void receive(float x,float y,float z) {
        if (remaining<0) owner.accept(this,x,y,z);
        else if (remaining==0 || !Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) owner.invalidate();
        else remaining--;
    }

    @Override public VertexConsumer addVertex(float x, float y, float z) {
        delegate.addVertex(x, y, z);
        receive(x,y,z);
        return this;
    }

    @Override public void addVertex(float x, float y, float z, int color, float u, float v,
                                    int overlay, int light, float nx, float ny, float nz) {
        delegate.addVertex(x, y, z, color, u, v, overlay, light, nx, ny, nz);
        receive(x,y,z);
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
