package perfecthitbox;

/** Reusable during refit. Expand slabs slightly to keep edge and zero-thickness hits. */
final class Bounds {
    private double x0, y0, z0, x1, y1, z1;

    Bounds() { reset(); }

    void reset() {
        x0 = y0 = z0 = Double.POSITIVE_INFINITY;
        x1 = y1 = z1 = Double.NEGATIVE_INFINITY;
    }

    void include(double[] p, int i) {
        double x=p[i], y=p[i+1], z=p[i+2];
        if (x<x0) x0=x;
        if (x>x1) x1=x;
        if (y<y0) y0=y;
        if (y>y1) y1=y;
        if (z<z0) z0=z;
        if (z>z1) z1=z;
    }

    int longestAxis() {
        return x1-x0 >= y1-y0 && x1-x0 >= z1-z0 ? 0 : y1-y0 >= z1-z0 ? 1 : 2;
    }

    void union(Bounds a, Bounds b) {
        x0=Math.min(a.x0,b.x0); y0=Math.min(a.y0,b.y0); z0=Math.min(a.z0,b.z0);
        x1=Math.max(a.x1,b.x1); y1=Math.max(a.y1,b.y1); z1=Math.max(a.z1,b.z1);
    }

    double near(Ray ray, double limit) {
        double start = 0, end = Math.min(ray.reach(), limit);
        Vec o=ray.origin(), d=ray.unitDirection();
        for (int i=0; i<3; i++) {
            double lo = i==0 ? x0 : i==1 ? y0 : z0;
            double hi = i==0 ? x1 : i==1 ? y1 : z1;
            double origin = i==0 ? o.x() : i==1 ? o.y() : o.z();
            double dir = i==0 ? d.x() : i==1 ? d.y() : d.z();
            if (hi < lo) return Double.POSITIVE_INFINITY;
            double margin = 1e-10 + 16 * Math.ulp(Math.max(Math.abs(origin), Math.max(Math.abs(lo), Math.abs(hi))));
            lo -= margin;
            hi += margin;
            if (dir == 0) {
                if (origin < lo || origin > hi) return Double.POSITIVE_INFINITY;
                continue;
            }
            double a = (lo-origin)/dir, b = (hi-origin)/dir;
            start = Math.max(start, Math.min(a,b));
            end = Math.min(end, Math.max(a,b));
            if (end < start) return Double.POSITIVE_INFINITY;
        }
        return start;
    }
}
