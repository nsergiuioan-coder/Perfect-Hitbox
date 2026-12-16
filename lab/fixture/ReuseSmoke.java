package perfecthitbox.client;

import org.joml.Matrix4f;
import perfecthitbox.*;
import java.util.Optional;
import java.lang.management.ManagementFactory;

/** Standalone check on the JDK 21 client classpath. No world or renderer required. */
public class ReuseSmoke {
    static final Vec ZERO=new Vec(0,0,0), FORWARD=new Vec(0,0,1);
    static final Ray RAY=new Ray(ZERO,FORWARD,16);
    static final Preload.Shape SQUARE=Preload.bake(new float[]{-1,-1,0,1,-1,0,1,1,0,-1,1,0},false);
    static final Matrix4f ID=new Matrix4f();
    static final Matrix4f M=new Matrix4f();
    static long calls() { return Preload.stats().get("queries"); }
    static void expect(boolean ok, String reason) { if(!ok)throw new AssertionError(reason); }

    static void repeat() {
        var f=new Preload.Frame(ID);
        f.add(SQUARE,M.translation(0,0,4),0);
        long before=calls();
        expect(f.first(ZERO,RAY,9).equals(Optional.of(new Hit(0,4))),"first hit");
        expect(f.first(new Vec(0,0,0),new Ray(ZERO,FORWARD,16),9).orElseThrow().distance()==4,"duplicate");
        expect(calls()==before+1,"same pose and ray traced twice");
        expect(f.first(ZERO,RAY,4).isEmpty(),"wall tie");
        expect(f.first(ZERO,RAY,4).isEmpty() && calls()==before+2,"duplicate miss was traced");
        expect(f.first(ZERO,RAY,5).isPresent(),"wall moved");
        expect(f.first(ZERO,new Ray(ZERO,FORWARD,Math.nextDown(4.0)),5).isEmpty(),"reach reduced");
        expect(f.first(ZERO,new Ray(ZERO,FORWARD,4),5).isPresent(),"reach endpoint");
        expect(f.first(new Vec(2,0,0),new Ray(ZERO,FORWARD,4),5).isEmpty(),"entity moved");
        expect(f.first(new Vec(2,0,0),new Ray(new Vec(2,0,0),FORWARD,4),5).isPresent(),"eye moved");
        expect(f.first(new Vec(2,0,0),new Ray(new Vec(2,0,0),new Vec(1,0,0),4),5).isEmpty(),"turn");
        f.first(ZERO,RAY,9);
        f.add(SQUARE,M.translation(0,0,2),0);
        expect(f.first(ZERO,RAY,9).orElseThrow().distance()==2,"added nearer draw");
        int[] tries={0};
        var callback=new Preload.Frame((o,r,w)->{
            if(++tries[0]==1)throw new IllegalArgumentException();
            return Optional.of(new Hit(1,3));
        });
        try { callback.first(ZERO,RAY,9);throw new AssertionError("ignored failure"); }
        catch(IllegalArgumentException expected) {}
        expect(callback.first(ZERO,RAY,9).isPresent(),"failed call cached");
        expect(callback.first(ZERO,RAY,9).isPresent() && tries[0]==2,"duplicate custom query");
    }

    static void cycle(int i) throws Exception {
        var cur=new Preload.Frame(ID);
        int n=(i&1)==0 ? 16 : 8;
        for(int p=n-1;p>=0;p--)cur.add(SQUARE,M.translation(p==n-1?0:20,0,p==n-1?i%5+1:8),0);
        // Any still-live matrices from another pose would affect the nearest face.
        expect(cur.first(ZERO,RAY,10).orElseThrow().distance()==i%5+1,"recycled stale transform");
        if ((Object)cur instanceof AutoCloseable snapshot) snapshot.close();
    }

    static void allocations() throws Exception {
        var held=new Preload.Frame(ID);
        held.add(SQUARE,M.translation(0,0,7),0);
        for(int i=0;i<4000;i++)cycle(i);
        var bean=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
        long bytes=bean.getCurrentThreadAllocatedBytes();
        for(int i=0;i<8000;i++)cycle(i);
        long cost=(bean.getCurrentThreadAllocatedBytes()-bytes)/8000;
        System.out.println("bytes per +12 draw snapshot and hit "+cost);
        expect(held.first(ZERO,RAY,9).orElseThrow().distance()==7,"modified live frame");
        expect(cost<1100,"too many bytes per pose "+cost);
    }
    public static void main(String[] args) throws Exception {
        if(args[0].equals("repeat")) repeat(); else allocations();
        System.out.println("OK "+args[0]);
    }
}
