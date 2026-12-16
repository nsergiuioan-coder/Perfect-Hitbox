package perfecthitbox;

import java.util.Optional;

public final class Direct {
    private Direct() {}

    /** Includes the reach endpoint, excludes the wall, resolves equal hits by face order. */
    public static Optional<Hit> first(Ray ray, Surface mesh, double wallDistance) {
        double best = exclusiveWallLimit(wallDistance);
        int closest = -1;
        for (int face = 0; face < mesh.faceCount(); face++) {
            double t = distance(ray, mesh, face);
            if (t >= 0 && t <= ray.reach() && t < best) {
                best = t;
                closest = face;
            }
        }
        return closest < 0 ? Optional.empty() : Optional.of(new Hit(closest, best));
    }

    /** Treat hits within four ULPs of a finite wall as ties, allowing for rounding in both distances. */
    public static double exclusiveWallLimit(double wallDistance) {
        return Double.isFinite(wallDistance) ? wallDistance - 4 * Math.ulp(wallDistance) : wallDistance;
    }

    /** Two-sided Möller–Trumbore. Returns the signed parameter or infinity on a miss. */
    static double distance(Ray ray, Surface mesh, int face) {
        double[] xyz = mesh.xyz();
        int[] indices = mesh.indices();
        int a = 3 * indices[3 * face];
        int b = 3 * indices[3 * face + 1];
        int c = 3 * indices[3 * face + 2];
        double ex = xyz[b] - xyz[a], ey = xyz[b+1] - xyz[a+1], ez = xyz[b+2] - xyz[a+2];
        double fx = xyz[c] - xyz[a], fy = xyz[c+1] - xyz[a+1], fz = xyz[c+2] - xyz[a+2];

        Vec d = ray.unitDirection();
        double px = d.y()*fz - d.z()*fy;
        double py = d.z()*fx - d.x()*fz;
        double pz = d.x()*fy - d.y()*fx;
        double det = ex*px + ey*py + ez*pz;
        if (det == 0) return Double.POSITIVE_INFINITY;

        Vec o = ray.origin();
        double x = o.x() - xyz[a], y = o.y() - xyz[a+1], z = o.z() - xyz[a+2];
        double u = (x*px + y*py + z*pz) / det;
        if (u < 0 || u > 1) return Double.POSITIVE_INFINITY;

        double qx = y*ez - z*ey, qy = z*ex - x*ez, qz = x*ey - y*ex;
        double v = (d.x()*qx + d.y()*qy + d.z()*qz) / det;
        if (v < 0 || u + v > 1) return Double.POSITIVE_INFINITY;
        return (fx*qx + fy*qy + fz*qz) / det;
    }
}
