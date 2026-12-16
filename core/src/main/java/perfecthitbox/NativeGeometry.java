package perfecthitbox;

import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/** Optional accelerator. A plain core.jar never needs a native library. */
public final class NativeGeometry {
    static final int MIN_FACES = 512;
    private static final String ACTIVE = "rust-avx2";
    private static final AtomicLong BOUNDS = new AtomicLong();
    private static final AtomicLong NEAREST = new AtomicLong();
    private static volatile String status = load();

    private NativeGeometry() {}

    public static boolean available() { return ACTIVE.equals(status); }
    public static String status() { return status; }
    public static long boundsCalls() { return BOUNDS.get(); }
    public static long nearestCalls() { return NEAREST.get(); }

    private static String load() {
        try {
            if (!Boolean.parseBoolean(System.getProperty("perfecthitbox.rust", "true"))) return "disabled";
            if (!System.getProperty("os.name").startsWith("Windows")
                    || !"amd64".equals(System.getProperty("os.arch"))) return "unsupported-platform";
            // The optional build embeds the digest in a sibling class. Never
            // search PATH, java.library.path or the working directory for code.
            var digestClass = Class.forName("perfecthitbox.RustDigest", false, NativeGeometry.class.getClassLoader());
            if (!Objects.equals(digestClass.getProtectionDomain().getCodeSource(),
                    NativeGeometry.class.getProtectionDomain().getCodeSource())) return "unexpected-source";
            var expected = (String) digestClass.getDeclaredField("SHA256").get(null);
            var sha = MessageDigest.getInstance("SHA-256");
            byte[] binary;
            try (var in = NativeGeometry.class.getResourceAsStream("perfecthitbox.dll")) {
                if (in == null) return "missing-library";
                binary = in.readNBytes(2 << 20);
                if (in.read() != -1 || !HexFormat.of().formatHex(sha.digest(binary)).equals(expected))
                    return "integrity-failure";
            }
            var directory = Files.createTempDirectory("perfecthitbox-");
            directory.toFile().deleteOnExit();
            var dll = directory.resolve("perfecthitbox.dll");
            Files.write(dll, binary, java.nio.file.StandardOpenOption.CREATE_NEW);
            dll.toFile().deleteOnExit();
            if (!HexFormat.of().formatHex(sha.digest(Files.readAllBytes(dll))).equals(expected))
                return "integrity-failure";
            System.load(dll.toAbsolutePath().toString());
            return probe() ? ACTIVE : "no-avx2";
        } catch (ClassNotFoundException absent) {
            return "java-only";
        } catch (Exception | LinkageError failure) {
            return "load-failure-" + failure.getClass().getSimpleName();
        }
    }

    static boolean bounds(Surface mesh, Bounds box) {
        if (!available() || mesh.xyz().length > 3*65536 || mesh.faceCount() > 16384) return false;
        double[] out = new double[6];
        try {
            if (!reduce(mesh.xyz(), out)) return false;
        } catch (LinkageError failure) {
            status = "bounds-unavailable";
            return false;
        }
        BOUNDS.incrementAndGet();
        box.include(out, 0);
        box.include(out, 3);
        return true;
    }

    static Optional<Hit> first(Ray ray, Surface mesh, double wallDistance) {
        if (!available()) return Direct.first(ray, mesh, wallDistance);
        Vec o = ray.origin(), d = ray.unitDirection();
        double[] distance = new double[1];
        try {
            int face = trace(mesh.xyz(), mesh.indices(), o.x(), o.y(), o.z(), d.x(), d.y(), d.z(),
                    ray.reach(), Direct.exclusiveWallLimit(wallDistance), distance);
            if (face == -2) return Optional.empty(); // Malformed indices.
            if (face < -2) return Direct.first(ray, mesh, wallDistance);
            NEAREST.incrementAndGet();
            return face == -1 ? Optional.empty() : Optional.of(new Hit(face, distance[0]));
        } catch (LinkageError failure) {
            status = "trace-unavailable";
            return Direct.first(ray, mesh, wallDistance);
        }
    }

    private static native boolean probe();
    private static native boolean reduce(double[] xyz, double[] result);
    private static native int trace(double[] xyz, int[] ids, double ox, double oy, double oz,
            double dx, double dy, double dz, double reach, double limit, double[] result);
}
