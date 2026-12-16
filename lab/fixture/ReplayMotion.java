import java.io.*;
import java.nio.file.*;
import perfecthitbox.Direct;
import perfecthitbox.Bvh;
import perfecthitbox.SurfaceIndex;
import perfecthitbox.Hit;
import perfecthitbox.Ray;
import perfecthitbox.Surface;
import perfecthitbox.Vec;

/** Offline batched queries against the exact doubles captured from the client. */
class ReplayMotion {
    private static Vec vector(DataInputStream data) throws IOException {
        return new Vec(data.readDouble(), data.readDouble(), data.readDouble());
    }

    private static Surface mesh(Path file) throws IOException {
        long size = Files.size(file);
        if (size == 0 || size % 72 != 0) throw new IOException("Incomplete mesh");
        double[] xyz = new double[Math.toIntExact(size / 8)];
        int[] indices = new int[xyz.length / 3];
        try (var in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            for (int i = 0; i < xyz.length; i++) xyz[i] = in.readDouble();
        }
        for (int i = 0; i < indices.length; i++) indices[i] = i;
        return new Surface(xyz, indices);
    }

    public static void main(String[] args) throws IOException {
        boolean dual = Boolean.getBoolean("dual");
        Bvh bvh = null;
        try (var in = new DataInputStream(new BufferedInputStream(System.in));
             var out = new DataOutputStream(new BufferedOutputStream(System.out))) {
            for (String file : args) {
                Surface surface = mesh(Path.of(file));
                var target = new SurfaceIndex.Target(new Vec(0,0,0), surface);
                if (dual) {
                    if (bvh == null) bvh = Bvh.build(surface);
                    else bvh.refit(surface);
                }
                int rays = in.readInt();
                for (int i = 0; i < rays; i++) {
                    var ray = new Ray(vector(in), vector(in), in.readDouble());
                    double wall = in.readDouble();
                    var hit = dual ? target.first(ray, wall) : Direct.first(ray, surface, wall);
                    out.writeDouble(hit.map(Hit::distance).orElse(Double.POSITIVE_INFINITY));
                    if (dual) {
                        var other = bvh.first(ray, wall);
                        out.writeDouble(other.map(Hit::distance).orElse(Double.POSITIVE_INFINITY));
                    }
                }
            }
        }
    }
}
