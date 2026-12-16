package perfecthitbox;

/** Conservative broad phase for two float-transformed boxes. The triangle
 * test remains responsible for endpoint and wall decisions. */
public final class BoxTest {
    private BoxTest() {}

    public static boolean mayHit(Ray ray, double wall, float x, float y, float z, float X, float Y, float Z) {
        double start = 0, end = Math.min(ray.reach(),wall);
        Vec o=ray.origin(), d=ray.unitDirection();
        for (int i=0;i<3;i++) {
            float lo=i==0?x:i==1?y:z, hi=i==0?X:i==1?Y:Z;
            if (!Float.isFinite(lo) || !Float.isFinite(hi) || hi<lo) return true;
            double pos=i==0?o.x():i==1?o.y():o.z(), dir=i==0?d.x():i==1?d.y():d.z();
            double margin=.001 + 32.0*Math.ulp(Math.max(Math.abs(lo),Math.abs(hi)));
            double a=lo-margin-pos, b=hi+margin-pos;
            if (dir==0) {
                if (a>0 || b<0) return false;
            } else {
                double u=a/dir, v=b/dir;
                start=Math.max(start,Math.min(u,v));
                end=Math.min(end,Math.max(u,v));
                if (end<start) return false;
            }
        }
        return true;
    }
}
