package perfecthitbox;

/** Packed XYZ triples and vertex-index triples. Buffers are shared and must remain read-only. */
public record Surface(double[] xyz, int[] indices) {
    public int faceCount() {
        return indices.length / 3;
    }
}
