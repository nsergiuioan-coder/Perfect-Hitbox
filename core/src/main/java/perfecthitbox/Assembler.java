package perfecthitbox;

import java.util.Arrays;
import java.util.List;

/** One stream per render pass. Never borrow vertices from a second pass. */
public final class Assembler {
    public enum Mode { TRIANGLES, QUADS }

    private final int width;
    private double[] xyz = new double[768];
    private int[] indices = new int[384];
    private int count, used;

    public Assembler(Mode mode) {
        width = switch (mode) {
            case TRIANGLES -> 3;
            case QUADS -> 4;
        };
    }

    public void accept(double x, double y, double z) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z))
            throw new IllegalArgumentException("Invalid vertex");
        int p = 3 * count;
        if (p == xyz.length) xyz = Arrays.copyOf(xyz, p * 2);
        xyz[p] = x;
        xyz[p+1] = y;
        xyz[p+2] = z;
        if (++count % width == 0) {
            int a = count - width;
            face(a, a+1, a+2);
            if (width == 4) face(a, a+2, a+3);
        }
    }

    private void face(int a, int b, int c) {
        int p = 3*a, q = 3*b, r = 3*c;
        double x = xyz[q]-xyz[p], y = xyz[q+1]-xyz[p+1], z = xyz[q+2]-xyz[p+2];
        double u = xyz[r]-xyz[p], v = xyz[r+1]-xyz[p+1], w = xyz[r+2]-xyz[p+2];
        if (x*v == y*u && x*w == z*u && y*w == z*v) return;
        if (used == indices.length) indices = Arrays.copyOf(indices, used * 2);
        indices[used++] = a;
        indices[used++] = b;
        indices[used++] = c;
    }

    public Surface finish() { return finish(List.of(this)); }

    /** Validate all streams before making the one packed copy. */
    public static Surface finish(List<Assembler> streams) {
        int vertices = 0, size = 0;
        for (Assembler stream : streams) {
            if (stream.count % stream.width != 0) throw new IllegalStateException("Partial primitive");
            vertices += stream.count;
            size += stream.used;
        }
        double[] positions = new double[3 * vertices];
        int[] faces = new int[size];
        int base = 0, offset = 0;
        for (Assembler stream : streams) {
            System.arraycopy(stream.xyz, 0, positions, 3 * base, 3 * stream.count);
            for (int i = 0; i < stream.used; i++) faces[offset++] = base + stream.indices[i];
            base += stream.count;
        }
        return new Surface(positions, faces);
    }
}
