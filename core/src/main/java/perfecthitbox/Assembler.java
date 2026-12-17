package perfecthitbox;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;

/** One stream per render pass. Never borrow vertices from a second pass. */
public final class Assembler {
    public enum Mode { TRIANGLES, QUADS }

    private final int width;
    private double[] xyz;
    private int[] indices;
    private int base, offset, capacity, slots, count, used;
    private boolean sealed;
    private boolean preserveSlots;

    /** Sizes only. Never cache coordinates, indices or entity references. */
    public static final class Layout {
        private final int[] vertices, faces;
        private int total, size;

        private Layout(List<Assembler> streams) {
            vertices = new int[streams.size()];
            faces = new int[streams.size()];
            for (int i=0; i<streams.size(); i++) {
                total += vertices[i] = streams.get(i).count;
                size += faces[i] = streams.get(i).used;
            }
        }
    }

    /** Write disjoint passes straight into the new surface when sizes are stable.
     * A changed stream can grow privately without affecting interleaved writes. */
    public static final class Batch {
        private final Layout hint;
        private final boolean preserveSlots;
        private final List<Assembler> streams = new ArrayList<>();
        private final double[] xyz;
        private final int[] indices;
        private int base, offset;
        private boolean sealed;

        public Batch(Layout hint) {
            this(hint,false);
        }

        /** Keep a collapsed primitive in its original slot during animation recording. */
        public Batch(Layout hint,boolean preserveSlots) {
            this.preserveSlots=preserveSlots;
            this.hint = hint;
            xyz = hint == null ? null : new double[3*hint.total];
            indices = hint == null ? null : new int[hint.size];
        }

        public Assembler open(Mode mode) {
            if (sealed) throw new IllegalStateException("Closed batch");
            int i = streams.size();
            Assembler stream;
            if (hint != null && i < hint.vertices.length) {
                stream = new Assembler(mode, xyz, indices, base, offset, hint.vertices[i], hint.faces[i]);
                base += hint.vertices[i];
                offset += hint.faces[i];
            } else stream = new Assembler(mode);
            stream.preserveSlots=preserveSlots;
            streams.add(stream);
            return stream;
        }

        public Layout layout() {
            return streams.size() > 32 ? null : new Layout(streams);
        }

        public Surface finish() {
            sealed = true;
            boolean exact = hint != null && streams.size() == hint.vertices.length;
            for (int i=0; i<streams.size(); i++) {
                Assembler s = streams.get(i);
                s.sealed = true;
                if (s.count % s.width != 0) throw new IllegalStateException("Partial primitive");
                exact = exact && s.count == hint.vertices[i] && s.used == hint.faces[i];
            }
            return exact ? new Surface(xyz, indices) : Assembler.finish(streams);
        }
    }

    public Assembler(Mode mode) {
        this(mode, new double[768], new int[384], 0, 0, 256, 384);
    }

    private Assembler(Mode mode, double[] xyz, int[] indices, int base, int offset, int capacity, int slots) {
        this.xyz = xyz;
        this.indices = indices;
        this.base = base;
        this.offset = offset;
        this.capacity = capacity;
        this.slots = slots;
        width = switch (mode) {
            case TRIANGLES -> 3;
            case QUADS -> 4;
        };
    }

    public void accept(double x, double y, double z) {
        if (sealed) throw new IllegalStateException("Closed stream");
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z))
            throw new IllegalArgumentException("Invalid vertex");
        if (count == capacity) grow();
        int p = 3 * (base + count);
        xyz[p] = x;
        xyz[p+1] = y;
        xyz[p+2] = z;
        if (++count % width == 0) {
            int a = base + count - width;
            face(a, a+1, a+2);
            if (width == 4) face(a, a+2, a+3);
        }
    }

    private void grow() {
        capacity = Math.max(16, 2*count);
        double[] larger = new double[3*capacity];
        System.arraycopy(xyz, 3*base, larger, 0, 3*count);
        xyz = larger;
        int[] local = new int[slots];
        for (int i=0; i<used; i++) local[i] = indices[offset+i]-base;
        indices = local;
        base = offset = 0;
    }

    private void face(int a, int b, int c) {
        if (!preserveSlots && collapsed(xyz,a,b,c)) return;
        append(a,b,c);
    }

    public static boolean collapsed(double[] xyz,int a,int b,int c) {
        int p = 3*a, q = 3*b, r = 3*c;
        double x = xyz[q]-xyz[p], y = xyz[q+1]-xyz[p+1], z = xyz[q+2]-xyz[p+2];
        double u = xyz[r]-xyz[p], v = xyz[r+1]-xyz[p+1], w = xyz[r+2]-xyz[p+2];
        return x*v == y*u && x*w == z*u && y*w == z*v;
    }
    private void append(int a,int b,int c) {
        if (used == slots) {
            slots = Math.max(12, 2*used);
            indices = Arrays.copyOfRange(indices, offset, offset+slots);
            offset = 0;
        }
        indices[offset+used++] = a;
        indices[offset+used++] = b;
        indices[offset+used++] = c;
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
            System.arraycopy(stream.xyz, 3 * stream.base, positions, 3 * base, 3 * stream.count);
            for (int i = 0; i < stream.used; i++)
                faces[offset++] = base + stream.indices[stream.offset+i] - stream.base;
            base += stream.count;
        }
        return new Surface(positions, faces);
    }
}
