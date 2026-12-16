package perfecthitbox.client;

import java.util.Random;
import org.joml.Matrix4f;
import perfecthitbox.*;

public final class FilterSmoke {
    static final Vec ZERO=new Vec(0,0,0), FORWARD=new Vec(0,0,1);
    static final Ray RAY=new Ray(ZERO,FORWARD,16);
    static final Preload.Shape SQUARE=Preload.bake(new float[]{-1,-1,0,1,-1,0,1,1,0,-1,1,0},false);
    static void expect(boolean ok,String name){if(!ok)throw new AssertionError(name);}

    public static void main(String[] args) {
        Vec origin=new Vec(7,0,5);
        Matrix4f inverse=new Matrix4f().translation(-7,0,-5);
        var f=new Preload.Frame(inverse);
        f.aim(origin,RAY);
        long empty=f.bytes();
        f.add(SQUARE,new Matrix4f().translation(7,0,5),0);
        expect(!f.empty() && f.bytes()==empty,"off-axis draw stored a matrix or lost READY");
        expect(f.first(origin,RAY,16).isEmpty(),"body");
        expect(!f.covers(origin,new Ray(new Vec(7,0,0),FORWARD,16)),"old pose reused after turn");
        try {
            f.first(origin,new Ray(new Vec(7,0,0),FORWARD,16),16);
            throw new AssertionError("partial geometry reported an authoritative result");
        } catch (IllegalStateException expected) {}
        System.setProperty("perfecthitbox.filter","false");
        Preload.startFrame();
        var off=new Preload.Frame(inverse);
        off.aim(origin,RAY);
        off.add(SQUARE,new Matrix4f().translation(7,0,5),0);
        expect(off.bytes()>empty && off.first(origin,new Ray(new Vec(7,0,0),FORWARD,16),16).isPresent(),"filter toggle");
        expect(!f.covers(origin,new Ray(new Vec(7,0,0),FORWARD,16)),"toggle invalidated guard");
        off.close();
        System.setProperty("perfecthitbox.filter","true");
        Preload.startFrame();
        expect(f.covers(origin,new Ray(new Vec(.1,0,0),FORWARD,16)),"small move");
        f.add(SQUARE,new Matrix4f().translation(0,0,4),0);
        expect(f.first(origin,RAY,16).orElseThrow().equals(new Hit(2,4)),"protrusion or face index");
        expect(f.first(origin,RAY,4).isEmpty(),"wall");
        var tap=new VertexTap(null,null,Assembler.Mode.QUADS,0);
        tap.stream=new Assembler(Assembler.Mode.QUADS);
        f.emit(java.util.List.of(tap));
        tap.stream.accept(-8,-1,-3);
        tap.stream.accept(-6,-1,-3);
        tap.stream.accept(-6,1,-3);
        tap.stream.accept(-8,1,-3);
        var mixed=new SurfaceIndex.Target(origin,tap.stream.finish());
        f.close();
        expect(f.restore(mixed.first(RAY,16).orElseThrow()).equals(new Hit(4,2)),"mixed raw nearest face");
        expect(!f.covers(origin,new Ray(new Vec(7,0,0),FORWARD,16)),"mixed guard lost on retirement");
        expect(f.restore(new Hit(1,3)).equals(new Hit(3,3)) && f.restore(null)==null,"mixed pass face offset");
        var edge=new Preload.Frame(inverse);
        edge.aim(origin,RAY);
        edge.add(SQUARE,new Matrix4f().translation(1,0,16),0);
        expect(edge.bytes()>empty && edge.first(origin,RAY,17).isPresent(),"touching ray at reach");
        edge.close();
        var ordered=new Preload.Frame(inverse);
        ordered.aim(origin,RAY);
        ordered.add(SQUARE,new Matrix4f().translation(7,0,5),1);
        ordered.add(SQUARE,new Matrix4f().translation(0,0,4),0);
        expect(ordered.first(origin,RAY,16).orElseThrow().face()==0,"pass order");
        var random=new Random(739);
        int omitted=0, hits=0;
        for(int i=0;i<20000;i++){
            float x=random.nextFloat(-24,24), y=random.nextFloat(-20,20), z=random.nextFloat(-8,32);
            var o=new Vec(x,y,z);
            var inv=new Matrix4f().translation(-x,-y,-z);
            if(i%11==0)inv.rotateY(.6f);
            var full=new Preload.Frame(inv);
            var test=new Preload.Frame(inv);
            double a=random.nextDouble(-.5,.5);
            var ray=new Ray(ZERO,new Vec(Math.sin(a),0,Math.cos(a)),i%2==0?12:20);
            test.aim(o,ray);
            for(int j=0;j<4;j++) {
                var m=new Matrix4f().translation(x,y,z);
                if(j==3)m.translation((float)(6*Math.sin(a)),0,(float)(6*Math.cos(a)));
                m.rotateXYZ(random.nextFloat(),random.nextFloat(),random.nextFloat()).scale(-2,3,.25f);
                full.add(SQUARE,m,0);test.add(SQUARE,m,0);
            }
            if(test.bytes()<full.bytes())omitted++;
            for(var r:new Ray[]{ray,RAY}){
                if(r==ray)expect(test.covers(o,r),"dropped current ray");
                if(test.covers(o,r)){
                    var ref=full.first(o,r,15);
                    if(ref.isPresent())hits++;
                    expect(ref.equals(test.first(o,r,15)),"trace mismatch "+i);
                }
            }
            full.close();test.close();
        }
        expect(omitted>8000 && hits>5000,"test did not exercise filter");
        System.out.println("OK filter 20000 poses, "+omitted+" trimmed, "+hits+" hits");
    }
}
