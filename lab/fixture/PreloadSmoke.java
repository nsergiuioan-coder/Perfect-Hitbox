package perfecthitbox.client;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import perfecthitbox.*;
import java.util.Random;
import java.util.List;
import java.util.UUID;
import java.lang.reflect.Proxy;
import com.mojang.blaze3d.vertex.VertexConsumer;

/** Run from an ordinary JVM on the mod compile classpath, without a game. */
public class PreloadSmoke {
    public record FakeVertex(Vector3f position) {}
    public record FakeFace(FakeVertex[] vertices) {}
    public record FakeCube(FakeFace[] quads) {}

    public static class CustomGeometry {
        public void createVerticesOfQuad() {}
    }

    private static void set(Capture capture,String name,Object value) throws Exception {
        var field=Capture.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(capture,value);
    }

    @SuppressWarnings("unchecked")
    private static void mixed(Preload.Shape shape, float[] xyz) throws Exception {
        var samples=new java.util.ArrayList<Capture.Sample>();
        Capture.observe(samples::add);
        var consumer=(VertexConsumer) Proxy.newProxyInstance(VertexConsumer.class.getClassLoader(),
                new Class<?>[]{VertexConsumer.class},(p,m,a)->p);
        var field=Capture.class.getDeclaredField("taps");
        field.setAccessible(true);
        for (int i=0;i<4;i++) {
            var capture=Capture.begin(UUID.randomUUID(),1);
            var taps=(List<VertexTap>)field.get(capture);
            var first=new VertexTap(consumer,capture,Assembler.Mode.QUADS,0);
            var second=new VertexTap(consumer,capture,Assembler.Mode.QUADS,1);
            taps.add(first); taps.add(second);
            second.begin(shape,new Matrix4f().translation(0,0,3),4);
            for (int j=0;j<(i==3?3:4);j++)
                second.addVertex(xyz[3*j],xyz[3*j+1],i==1?Float.NaN:i==2?Float.POSITIVE_INFINITY:3);
            second.end();
            for (int j=0;j<4;j++) first.addVertex(xyz[3*j],xyz[3*j+1],2);
            capture.publish(0);
        }
        // Simulate the output of the render-type filter without booting a GL context.
        // Single prepared, raw, mixed, extra non-skipped pass, unknown layer.
        for (int i=0;i<5;i++) {
            var capture=Capture.begin(UUID.randomUUID(),1);
            var tap=new VertexTap(consumer,capture,Assembler.Mode.QUADS,-1);
            set(capture,"provisional",tap);
            set(capture,"nonSkipped",1);
            var passField=Capture.class.getDeclaredField("passes");
            passField.setAccessible(true);
            ((List<String>)passField.get(capture)).add("entity_translucent/AMBIGUOUS");
            if (i!=1) {
                tap.begin(shape,new Matrix4f().translation(0,0,3),4);
                for (int j=0;j<4;j++) tap.addVertex(xyz[3*j],xyz[3*j+1],3);
                tap.end();
            }
            if (i==1 || i==2) for (int j=0;j<4;j++) tap.addVertex(xyz[3*j],xyz[3*j+1],2);
            if (i==3) set(capture,"nonSkipped",2);
            if (i==4) set(capture,"ambiguous",true);
            capture.publish(0);
        }
        Capture.observe(null);
        if (samples.size()!=9 || samples.getFirst().invalid()) throw new AssertionError();
        for (int i=1;i<4;i++) if (!samples.get(i).invalid()) throw new AssertionError("case "+i);
        if (samples.get(4).ambiguous() || samples.get(4).surface().orElseThrow().faceCount()!=2)
            throw new AssertionError("prepared translucent");
        for (int i=5;i<9;i++)
            if (!samples.get(i).ambiguous() || samples.get(i).surface().isPresent())
                throw new AssertionError("unsafe translucent promotion "+i);
        var output=samples.getFirst().surface().orElseThrow();
        if (output.faceCount()!=4 || output.xyz()[2]!=2 || output.xyz()[14]!=3)
            throw new AssertionError("mixed pass order");
    }

    public static void main(String[] args) throws Exception {
        if (Preload.enabled()!=Boolean.parseBoolean(args[0])) throw new AssertionError();
        float[] xyz={-1,-1,0, 1,-1,0, 1,1,0, -1,1,0};
        var shape=Preload.bake(xyz,false);
        var vertices=new FakeVertex[4];
        for (int i=0;i<4;i++) vertices[i]=new FakeVertex(new Vector3f(xyz[3*i],xyz[3*i+1],0));
        var geo=Preload.geo(new FakeCube(new FakeFace[]{null,new FakeFace(vertices)}));
        if (geo==null || Preload.geo(new Object())!=null) throw new AssertionError();
        var zero=new Vec(0,0,0);
        var ray=new Ray(zero,new Vec(0,0,1),2);
        var frame=new Preload.Frame(new Matrix4f().translation(0,0,-1));
        var pose=new Matrix4f().translation(0,0,3);
        frame.add(shape,pose,0);
        frame.add(geo,pose,0);
        pose.identity();
        if (!frame.first(zero,ray,3).orElseThrow().equals(new Hit(0,2))) throw new AssertionError();
        if (frame.first(zero,ray,2).isPresent()) throw new AssertionError();
        var reordered=new Preload.Frame(new Matrix4f());
        reordered.add(shape,new Matrix4f().translation(0,0,2),1);
        reordered.add(shape,new Matrix4f().translation(20,0,2),0);
        reordered.add(shape,new Matrix4f().translation(0,0,2),0);
        if (!reordered.first(zero,ray,3).orElseThrow().equals(new Hit(2,2)))
            throw new AssertionError("prepared pass order or tie");
        if (Preload.stockQuads(new CustomGeometry())) throw new AssertionError("non-stock vertices");
        if (Preload.enabled()) mixed(shape,xyz);
        Preload.register(new Preload.Adapter() {
            public Preload.Prepared prepare(net.minecraft.client.renderer.entity.EntityRenderer<?> renderer,
                                            net.minecraft.world.entity.Entity entity, float dt) {
                throw new AssertionError("missing dispatch matrix");
            }
            public Preload.Prepared prepare(net.minecraft.client.renderer.entity.EntityRenderer<?> renderer,
                                            net.minecraft.world.entity.Entity entity, float dt, Matrix4f dispatch) {
                if (dt==.25f && dispatch.m30()!=42) throw new AssertionError("wrong matrix");
                dispatch.identity();
                return null;
            }
        });
        var dispatch=new Matrix4f().translation(42,0,0);
        Preload.prepare(null,null,.25f,dispatch);
        if (dispatch.m30()!=42) throw new AssertionError("renderer matrix mutated");
        Preload.register((renderer, entity, dt) -> {
            if (dt<0) throw new IllegalStateException("unsupported");
            return (origin,r,w) -> java.util.Optional.of(new Hit(0,2));
        });
        if (Preload.prepare(null,null,-1)!=null) throw new AssertionError();
        var adapted=Preload.prepare(null,null,.5f);
        if (Preload.enabled()!=(adapted!=null)) throw new AssertionError();
        if (adapted!=null) {
            var custom=new Preload.Frame(adapted);
            if (custom.first(zero,ray,2).isPresent() ||
                !custom.first(zero,ray,3).orElseThrow().equals(new Hit(0,2))) throw new AssertionError();
        }
        var rng=new Random(41921);
        int hits=0;
        for (int i=0;i<2000;i++) {
            var f=new Preload.Frame(new Matrix4f());
            var s=new Assembler(Assembler.Mode.QUADS);
            for (int j=0;j<3;j++) {
                var p=new Matrix4f().translation(rng.nextFloat()*4-2,rng.nextFloat()*4-2,rng.nextFloat()*4)
                    .rotateXYZ(rng.nextFloat(),rng.nextFloat(),rng.nextFloat())
                    .scale(j==0?-1:1,1,.75f);
                f.add(j==1?geo:shape,p,0);
                for (var vertex:vertices) {
                    var q=p.transformPosition(vertex.position(),new Vector3f());
                    s.accept(q.x,q.y,q.z);
                }
            }
            double wall=i%3==0?1:3;
            var expected=Direct.first(ray,s.finish(),wall);
            if (!f.first(zero,ray,wall).equals(expected)) throw new AssertionError("case "+i);
            if (expected.isPresent()) hits++;
        }
        if (hits<100 || hits>1900) throw new AssertionError("random coverage");
        System.out.println("2000 exact matches, "+hits+" hits");
        System.out.println("OK "+Preload.enabled()+" "+Preload.stats());
    }
}
