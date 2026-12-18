package perfecthitbox.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.*;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import perfecthitbox.*;

/** Model-owned snapshots. No map of models, entities or class loaders survives a reload. */
public final class Preload {
    private static final boolean ENABLED = Boolean.parseBoolean(System.getProperty("perfecthitbox.preload","true"));
    private static final LongAdder MODEL = new LongAdder(), GEO = new LongAdder(), ERRORS = new LongAdder();
    private static long models, geos, prepared, mixed, fallback, materialized, queries, reloads, custom, translucent;
    private static long reusedQueries, reusedBuffers, skippedMatrices, fullySkipped, uncovered;
    private static boolean filter = filterEnabled();
    private static boolean filterEnabled() {
        return Boolean.parseBoolean(System.getProperty("perfecthitbox.filter","true"));
    }
    // Sample once per render frame. Existing snapshots always keep their own bounds.
    static void startFrame() { filter=filterEnabled(); }
    private static final List<Adapter> ADAPTERS = new CopyOnWriteArrayList<>();

    /** Return null unless the entire visible body is covered by this adapter. */
    @FunctionalInterface public interface Adapter {
        Prepared prepare(EntityRenderer<?> renderer, Entity entity, float partial);
        /** Opt in only when the pose can be sampled without invoking the renderer. */
        default Placed atClick(EntityRenderer<?> renderer, Entity entity, Vec eye) { return null; }
        default Prepared prepare(EntityRenderer<?> renderer, Entity entity, float partial, Matrix4f dispatch) {
            return prepare(renderer,entity,partial);
        }
        default void reload() {}
    }

    public record Placed(Vec origin, Prepared pose) {
        public Placed {
            Objects.requireNonNull(origin);
            Objects.requireNonNull(pose);
        }
    }

    static Placed atClick(EntityRenderer<?> renderer,Entity entity,Vec eye) {
        for (Adapter adapter:ADAPTERS) {
            Placed placed=adapter.atClick(renderer,entity,eye);
            if (placed!=null) return placed;
        }
        return null;
    }

    /** Snapshot of one pose. Never read a later entity state in first(). */
    @FunctionalInterface public interface Prepared {
        Optional<Hit> first(Vec origin, Ray ray, double wallDistance);
    }

    public static void register(Adapter adapter) {
        ADAPTERS.add(Objects.requireNonNull(adapter));
    }

    static boolean hasAdapters() { return ENABLED && !ADAPTERS.isEmpty(); }

    static Prepared prepare(EntityRenderer<?> renderer, Entity entity, float partial) {
        return prepare(renderer,entity,partial,new Matrix4f());
    }

    static Prepared prepare(EntityRenderer<?> renderer, Entity entity, float partial, Matrix4f dispatch) {
        if (!hasAdapters()) return null;
        for (Adapter adapter : ADAPTERS) {
            try {
                Prepared pose=adapter.prepare(renderer,entity,partial,new Matrix4f(dispatch));
                if (pose!=null) return pose;
            } catch (RuntimeException | LinkageError error) {
                failed();
                return null;
            }
        }
        return null;
    }
    private Preload() {}
    public static boolean enabled() { return ENABLED; }
    /** The bake counters may be updated by resource workers. Draw counters belong to the render thread. */
    public static Map<String,Long> stats() {
        return Map.ofEntries(Map.entry("modelBaked",MODEL.sum()), Map.entry("geoBaked",GEO.sum()),
            Map.entry("bakeErrors",ERRORS.sum()), Map.entry("modelDraws",models), Map.entry("geoDraws",geos),
            Map.entry("prepared",prepared), Map.entry("mixed",mixed), Map.entry("fallback",fallback),
            Map.entry("materialized",materialized), Map.entry("queries",queries), Map.entry("reloads",reloads),
            Map.entry("custom",custom), Map.entry("translucent",translucent),
            Map.entry("reusedQueries",reusedQueries), Map.entry("reusedBuffers",reusedBuffers),
            Map.entry("skippedMatrices",skippedMatrices), Map.entry("fullySkipped",fullySkipped),
            Map.entry("uncovered",uncovered));
    }
    static void translucent() { translucent++; }
    static void reload() {
        reloads++;
        for (Adapter adapter:ADAPTERS) {
            try { adapter.reload(); }
            catch (RuntimeException | LinkageError error) { failed(); }
        }
    }
    static void report(boolean used, boolean raw, boolean output) {
        if (used && !raw) { prepared++; if (output) materialized++; }
        else if (used) mixed++;
        else if (raw) fallback++;
    }
    public static void failed() { ERRORS.increment(); }
    public interface Baked { Shape perfecthitbox$getShape(); }

    // A renderer subclass can override vertex emission without changing the
    // number of vertices. Resolve that once per class, without linking GeckoLib.
    private static final ClassValue<Boolean> STOCK_QUADS = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            try {
                boolean found=false;
                for (var method:type.getMethods()) {
                    if (!method.getName().equals("createVerticesOfQuad")) continue;
                    if (!method.isDefault() || !method.getDeclaringClass().getName()
                            .equals("software.bernie.geckolib.renderer.GeoRenderer")) return false;
                    found=true;
                }
                return found;
            } catch (RuntimeException | LinkageError incompatible) {
                return false;
            }
        }
    };
    public static boolean stockQuads(Object renderer) { return STOCK_QUADS.get(renderer.getClass()); }

    public static final class Shape {
        private final Surface mesh;
        double[] vertices(){return mesh.xyz();}
        boolean bounded(Matrix4f m,float x,float y,float z){
            // Same physical coordinate bound as VisualAlignment.valid.
            // 180 * sqrt(2) stays inside the bound after undoing entity yaw.
            return Math.abs(m.m30()-x)+rx*Math.abs(m.m00())+ry*Math.abs(m.m10())+rz*Math.abs(m.m20())<=180 &&
                   Math.abs(m.m31()-y)+rx*Math.abs(m.m01())+ry*Math.abs(m.m11())+rz*Math.abs(m.m21())<=255 &&
                   Math.abs(m.m32()-z)+rx*Math.abs(m.m02())+ry*Math.abs(m.m12())+rz*Math.abs(m.m22())<=180;
        }
        private final boolean geo;
        private final float rx, ry, rz;
        private final Vector3f lo = new Vector3f(Float.POSITIVE_INFINITY);
        private final Vector3f hi = new Vector3f(Float.NEGATIVE_INFINITY);
        Shape(float[] xyz, boolean geo) {
            this.geo = geo;
            var stream = new Assembler(Assembler.Mode.QUADS);
            var p = new Vector3f();
            for (int i=0; i<xyz.length; i+=3) {
                p.set(xyz[i],xyz[i+1],xyz[i+2]);
                lo.min(p); hi.max(p);
                stream.accept(p.x,p.y,p.z);
            }
            mesh = stream.finish();
            rx=Math.max(Math.abs(lo.x),Math.abs(hi.x));
            ry=Math.max(Math.abs(lo.y),Math.abs(hi.y));
            rz=Math.max(Math.abs(lo.z),Math.abs(hi.z));
        }
    }

    public static Shape bake(float[] xyz, boolean geo) {
        if (xyz.length == 0) return null;
        var shape = new Shape(xyz, geo);
        (geo ? GEO : MODEL).increment();
        return shape;
    }

    /** Reflection is restricted to public record accessors and never runs in the query loop. */
    public static Shape geo(Object cube) {
        try {
            var faces = (Object[]) cube.getClass().getMethod("quads").invoke(cube);
            float[] xyz = new float[faces.length * 12];
            int i = 0;
            for (var face : faces) {
                if (face == null) continue;
                var vertices = (Object[]) face.getClass().getMethod("vertices").invoke(face);
                if (vertices.length != 4) throw new IllegalArgumentException();
                for (var vertex : vertices) {
                    var p = (Vector3f) vertex.getClass().getMethod("position").invoke(vertex);
                    xyz[i++] = p.x; xyz[i++] = p.y; xyz[i++] = p.z;
                }
            }
            return bake(Arrays.copyOf(xyz,i), true);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            failed();
            return null;
        }
    }

    /** Only these two consumers can participate in begin/end. Ordinary
     * drawing can bypass all capture state, including third-party sinks. */
    public static boolean recording(VertexConsumer sink){
        return (sink instanceof VertexTap || sink instanceof ClickGeometry.Sink) &&
                (ClickGeometry.sampling() || Capture.tracking());
    }

    public static void begin(VertexConsumer sink, Shape shape, Matrix4f pose) {
        if (ENABLED && shape != null && sink instanceof VertexTap tap && tap.mode == Assembler.Mode.QUADS &&
                pose.isFinite() && pose.isAffine() && pose.determinant3x3()!=0) {
            tap.begin(shape,pose,shape.mesh.xyz().length/3);
        } else if (ENABLED && shape!=null && sink instanceof ClickGeometry.Sink click &&
                pose.isFinite() && pose.isAffine() && pose.determinant3x3()!=0) {
            click.begin(shape.mesh.xyz().length/3);
        }
    }
    public static void end(VertexConsumer sink) {
        if (sink instanceof VertexTap tap) tap.end();
        else if (sink instanceof ClickGeometry.Sink click) click.end();
    }

    // Only the client render thread owns these buffers. Snapshot retirement
    // releases all model references before the storage can be reused.
    private static final ArrayDeque<Draw[]> buffers = new ArrayDeque<>();
    private static final class Draw {
        final Matrix4f pose = new Matrix4f();
        Shape shape;
        int pass;
    }
    static void clearBuffers() { buffers.clear(); }

    /** A frame owns only fixed poses and references to immutable model geometry. */
    static final class Frame implements AutoCloseable {
        private Draw[] draws;
        private int size;
        private boolean outOfOrder, closed, hasFaces;
        private Vec lastOrigin;
        private Ray lastRay;
        private double lastWall;
        private Optional<Hit> lastResult;
        private final Matrix4f inverse;
        private final Prepared adapterPose;
        private int side, omittedFaces;
        private double limit, extent=Double.NEGATIVE_INFINITY;
        Frame(Matrix4f inverse) { this.inverse=inverse; adapterPose=null; }
        Frame(Prepared pose) { this.inverse=null; adapterPose=pose; custom++; }

        // Signed distance to the nearest end of the segment along each axis.
        // The entity origin only chooses a cheap test, never a bound on the model.
        private static double gap(double start,double delta) {
            double end=start+delta;
            return start>0 ? Math.max(0,Math.min(start,end)) : Math.min(0,Math.max(start,end));
        }
        void aim(Vec origin,Ray ray) {
            if (!filter || (inverse.properties() & Matrix4f.PROPERTY_TRANSLATION)==0) return;
            Vec p=ray.origin(), d=ray.unitDirection();
            double x=gap(p.x()-origin.x(),d.x()*ray.reach());
            double y=gap(p.y()-origin.y(),d.y()*ray.reach());
            double z=gap(p.z()-origin.z(),d.z()*ray.reach());
            int axis=Math.abs(x)>=Math.abs(y) ? 1 : 2;
            double best=axis==1 ? x : y;
            if (Math.abs(z)>Math.abs(best)) { axis=3; best=z; }
            if (Math.abs(best)>.01) {
                side=best<0 ? -axis : axis;
                limit=Math.abs(best);
            }
        }
        private boolean outside(Shape s, Matrix4f m) {
            double a,b,c,t,offset;
            switch (Math.abs(side)) {
                case 1 -> { a=m.m00(); b=m.m10(); c=m.m20(); t=m.m30(); offset=inverse.m30(); }
                case 2 -> { a=m.m01(); b=m.m11(); c=m.m21(); t=m.m31(); offset=inverse.m31(); }
                default -> { a=m.m02(); b=m.m12(); c=m.m22(); t=m.m32(); offset=inverse.m32(); }
            }
            // Support of a symmetric box containing the baked vertices. Inflate
            // before cancellation to cover both float transforms, even at scale.
            double r=Math.abs(a)*s.rx+Math.abs(b)*s.ry+Math.abs(c)*s.rz;
            double magnitude=r+Math.abs(t)+Math.abs(offset);
            double bound=(side<0 ? -(t+offset) : t+offset)+r+.001+1e-5*magnitude;
            if (!(magnitude<Float.MAX_VALUE/2 && bound<limit)) return false;
            extent=Math.max(extent,bound);
            return true;
        }
        boolean trimmed() { return omittedFaces!=0; }
        boolean covers(Vec origin,Ray ray) {
            if (!trimmed()) return true;
            Vec p=ray.origin(), d=ray.unitDirection();
            double start,dir;
            switch (Math.abs(side)) {
                case 1 -> { start=p.x()-origin.x(); dir=d.x(); }
                case 2 -> { start=p.y()-origin.y(); dir=d.y(); }
                default -> { start=p.z()-origin.z(); dir=d.z(); }
            }
            double end=start+dir*ray.reach();
            if ((side<0 ? -Math.max(start,end) : Math.min(start,end))>extent) return true;
            uncovered++;
            return false;
        }
        Hit restore(Hit hit) {
            return hit==null || !trimmed() ? hit : new Hit(omittedFaces+hit.face(),hit.distance());
        }
        void add(Shape shape, Matrix4f pose, int pass) {
            if (closed) throw new IllegalStateException("Retired frame");
            lastResult=null;
            if (shape.geo) geos++; else models++;
            hasFaces |= shape.mesh.faceCount()>0;
            // Only a contiguous prefix of pass zero can be removed without
            // changing later pass order, including a switch to raw vertices.
            if (size==0 && side!=0 && pass==0 && shape.mesh.faceCount()>0 && outside(shape,pose)) {
                omittedFaces+=shape.mesh.faceCount();
                skippedMatrices++;
                return;
            }
            if (draws==null) {
                draws=buffers.pollFirst();
                if (draws==null) draws=new Draw[16];
                else reusedBuffers++;
            }
            if (size==draws.length) draws=Arrays.copyOf(draws,2*size);
            if (size>0 && pass<draws[size-1].pass) outOfOrder=true;
            Draw draw=draws[size];
            if (draw==null) draws[size]=draw=new Draw();
            draw.pose.set(pose);
            draw.shape=shape;
            draw.pass=pass;
            size++;
        }
        long bytes() { return 280L + 160L*size; }
        boolean empty() { return adapterPose==null && !hasFaces; }
        @Override public void close() {
            if (closed) return;
            closed=true;
            if (draws!=null && draws.length<=128 && buffers.size()<512) {
                for (int i=0;i<size;i++) draws[i].shape=null;
                buffers.addLast(draws);
            }
            draws=null;
            size=0;
        }

        // Match the two float transforms of the renderer and Capture.accept separately.
        private void transform(Draw draw, Assembler stream, double[] target) {
            double[] local = draw.shape.mesh.xyz();
            var p = new Vector3f();
            Matrix4f m = inverse;
            for (int i=0;i<local.length;i+=3) {
                draw.pose.transformPosition((float)local[i], (float)local[i+1], (float)local[i+2], p);
                float x=m.m00()*p.x+m.m10()*p.y+m.m20()*p.z+m.m30();
                float y=m.m01()*p.x+m.m11()*p.y+m.m21()*p.z+m.m31();
                float z=m.m02()*p.x+m.m12()*p.y+m.m22()*p.z+m.m32();
                if (stream!=null) stream.accept(x,y,z);
                else { target[i]=x; target[i+1]=y; target[i+2]=z; }
            }
        }
        void emit(List<VertexTap> passes) {
            for (int i=0;i<size;i++) {
                var draw=draws[i];
                transform(draw,passes.get(draw.pass).stream,null);
            }
        }
        Optional<Hit> first(Vec origin, Ray world, double wall) {
            if (closed) throw new IllegalStateException("Retired frame");
            // Scoped to this immutable pose only. Even a one-ULP reach or wall
            // change must go through the full intersection path.
            if (lastResult!=null && lastWall==wall && origin.equals(lastOrigin) && world.equals(lastRay)) {
                reusedQueries++;
                return lastResult;
            }
            if (!covers(origin,world)) throw new IllegalStateException("Ray outside retained pose");
            Optional<Hit> result=trace(origin,world,wall);
            lastOrigin=origin;
            lastRay=world;
            lastWall=wall;
            return lastResult=result;
        }
        private Optional<Hit> trace(Vec origin, Ray world, double wall) {
            queries++;
            if (adapterPose!=null) {
                return adapterPose.first(origin,world,wall).filter(hit ->
                    hit.face()>=0 && hit.distance()>=0 && hit.distance()<=world.reach()
                        && hit.distance()<Direct.exclusiveWallLimit(wall));
            }
            if (size==0) {
                if (trimmed() && lastResult==null) fullySkipped++;
                return Optional.empty();
            }
            Vec o=world.origin();
            // Assembler concatenates passes in buffer-request order. Stable
            // sorting preserves emission order inside each pass on ties.
            if (outOfOrder) {
                Arrays.sort(draws,0,size,Comparator.comparingInt(draw -> draw.pass));
                outOfOrder=false;
            }
            var ray=new Ray(new Vec(o.x()-origin.x(),o.y()-origin.y(),o.z()-origin.z()),
                    world.unitDirection(),world.reach());
            Hit best=null;
            int base=omittedFaces;
            var a=new Vector3f(); var b=new Vector3f();
            var lo=new Vector3f(); var hi=new Vector3f();
            for (int i=0;i<size;i++) {
                var draw=draws[i];
                Shape shape=draw.shape;
                draw.pose.transformAab(shape.lo,shape.hi,a,b);
                inverse.transformAab(a,b,lo,hi);
                if (BoxTest.mayHit(ray,wall,lo.x,lo.y,lo.z,hi.x,hi.y,hi.z)) {
                    var xyz=new double[shape.mesh.xyz().length];
                    transform(draw,null,xyz);
                    Hit hit=Direct.first(ray,new Surface(xyz,shape.mesh.indices()),wall).orElse(null);
                    if (hit!=null && (best==null || hit.distance()<best.distance()))
                        best=new Hit(base+hit.face(),hit.distance());
                }
                base+=shape.mesh.faceCount();
            }
            return Optional.ofNullable(best);
        }
    }
}
