import java.util.*;
import perfecthitbox.*;

/** Source-file launch, with the shipped JAR as the only class path entry. */
class GeometryCheck {
    static final Vec ZERO = new Vec(0,0,0);
    static final Vec FORWARD = new Vec(0,0,1);
    static final double INF = Double.POSITIVE_INFINITY;
    static int checks;

    static void check(boolean ok) {
        if (!ok) throw new AssertionError("check " + checks + " failed, " + NativeGeometry.status());
        checks++;
    }

    static Surface plane(int faces) {
        int[] ids = new int[faces*3];
        for (int i=0; i<ids.length; i++) ids[i] = i%3;
        return new Surface(new double[]{-1,-1,2, 1,-1,2, 0,1,2}, ids);
    }

    public static void main(String[] args) {
        boolean rust = args[0].equals("rust-avx2");
        System.out.println(NativeGeometry.status());
        check(args[0].equals(NativeGeometry.status()));
        var center = new Ray(ZERO, FORWARD, 2);
        var small = new SurfaceIndex.Target(ZERO, plane(511));
        check(small.first(center, INF).orElseThrow().equals(new Hit(0,2)));
        check(NativeGeometry.boundsCalls() == 0 && NativeGeometry.nearestCalls() == 0);
        var target = new SurfaceIndex.Target(ZERO, plane(512));
        check(target.first(new Ray(new Vec(2,0,0), FORWARD, 3), INF).isEmpty());
        check(NativeGeometry.boundsCalls() == (rust ? 1 : 0) && NativeGeometry.nearestCalls() == 0);
        check(target.first(center, INF).orElseThrow().equals(new Hit(0,2)));
        check(target.first(center, 2).isEmpty());
        check(target.first(center, 2+4*Math.ulp(2.0)).isEmpty());
        check(target.first(center, 2+5*Math.ulp(2.0)).isPresent());
        check(target.first(new Ray(ZERO, FORWARD, Math.nextDown(2.0)), INF).isEmpty());
        check(target.first(new Ray(new Vec(0,1,4), new Vec(0,0,-1), 2), INF).isPresent());
        check(target.first(new Ray(new Vec(0,0,2), FORWARD, 0), INF).isPresent());
        check(NativeGeometry.nearestCalls() == (rust ? 7 : 0));
        Vec shift = new Vec(1e6,-1e6,0);
        check(new SurfaceIndex.Target(shift, plane(512)).first(new Ray(shift, FORWARD, 2), INF)
                .orElseThrow().equals(new Hit(0,2)));
        Random rng = new Random(90125);
        int positives = 0;
        for (int vertices : new int[]{3,4,5,6,7,1280,1281,1282,1283,41312}) {
            double[] xyz = rng.doubles(3*vertices,-2,2).toArray();
            int[] ids = rng.ints(3*(vertices > 2000 ? 10328 : 513),0,vertices).toArray();
            Surface mesh = new Surface(xyz, ids);
            var randomTarget = new SurfaceIndex.Target(ZERO, mesh);
            long before = NativeGeometry.nearestCalls();
            for (int i=0; i<500; i++) {
                double x = rng.nextDouble()-.5, y = rng.nextDouble()-.5;
                Vec unit = new Vec(x, y, Math.sqrt(1-x*x-y*y));
                var ray = new Ray(new Vec(0,0,-3), unit, i%3==0 ? 2 : 5);
                double wall = i%2==0 ? INF : 2.5;
                var ref = Direct.first(ray, mesh, wall);
                if (ref.isPresent()) positives++;
                check(ref.equals(randomTarget.first(ray, wall)));
            }
            if (rust && vertices > 100) check(NativeGeometry.nearestCalls() > before);
        }
        check(positives > 1000);
        check(NativeGeometry.boundsCalls() == (rust ? 12 : 0));
        check(args[0].equals(NativeGeometry.status()));
        long calls = NativeGeometry.nearestCalls();
        var excessive = new SurfaceIndex.Target(ZERO, plane(16385));
        check(excessive.first(center, INF).orElseThrow().equals(new Hit(0,2)));
        double[] oversized = Arrays.copyOf(plane(1).xyz(), 65537*3);
        var large = new SurfaceIndex.Target(ZERO, new Surface(oversized, plane(512).indices()));
        check(large.first(center, INF).orElseThrow().equals(new Hit(0,2)));
        check(NativeGeometry.boundsCalls() == (rust ? 12 : 0));
        check(NativeGeometry.nearestCalls() == calls);
        if (rust) {
            var broken = plane(512);
            broken.indices()[broken.indices().length-1] = -1;
            var malformed = new SurfaceIndex.Target(ZERO, broken);
            check(malformed.first(center, INF).isEmpty());
            check(NativeGeometry.nearestCalls() == calls);
        }
        check(rust == NativeGeometry.available());
        System.out.printf("OK %d checks, %d/5000 positive, bounds=%d nearest=%d%n",
                checks, positives, NativeGeometry.boundsCalls(), NativeGeometry.nearestCalls());
    }
}
