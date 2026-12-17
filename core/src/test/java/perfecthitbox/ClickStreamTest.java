package perfecthitbox;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import java.util.*;

class ClickStreamTest {
    static final Ray R=new Ray(new Vec(0,0,0),new Vec(0,0,1),16);

    @Test void orderWallAndDegenerate() {
        var streams=new ClickStream(R,17);
        var first=streams.open(Assembler.Mode.QUADS);
        var second=streams.open(Assembler.Mode.TRIANGLES);
        second.accept(-1,-1,16);second.accept(1,-1,16);second.accept(0,1,16);
        first.accept(-1,-1,16);first.accept(1,-1,16);first.accept(1,1,16);first.accept(-1,1,16);
        assertEquals(new Hit(0,16),streams.hit());
        assertEquals(3,streams.faces());
        var blocked=new ClickStream(R,16);
        var p=blocked.open(Assembler.Mode.QUADS);
        p.accept(-1,-1,16);p.accept(1,-1,16);p.accept(0,1,16);p.accept(0,1,16);
        assertNull(blocked.hit());
        assertEquals(1,blocked.faces());
    }

    @Test void failOnPartialOrInvalid() {
        var bad=new ClickStream(R,20);
        var p=bad.open(Assembler.Mode.TRIANGLES);
        p.accept(1,2,3);
        assertThrows(IllegalStateException.class,bad::hit);
        assertThrows(IllegalArgumentException.class,()->p.accept(Double.NaN,1,2));
    }

    @Test void localTriangleIsDetachedAndMustIntersectTheReceivingRay() {
        var stream=new ClickStream(R,17,true);
        var pass=stream.open(Assembler.Mode.TRIANGLES);
        pass.accept(-1,-1,4);pass.accept(1,-1,4);pass.accept(0,1,4);
        var face=stream.localFace(0,0,-1);
        pass.accept(-1,-1,2);pass.accept(1,-1,2);pass.accept(0,1,2);
        assertEquals(3,face.distance(R));
        assertEquals(2,stream.localFace(0,0,0).distance(R));
        assertTrue(face.withinBounds(1,1));
        assertFalse(face.withinBounds(.1,1));
        assertFalse(face.withinBounds(1,0));
        assertFalse(stream.localFace(Double.NaN,0,0).withinBounds(1,1));
        assertEquals(Double.POSITIVE_INFINITY,face.distance(new Ray(R.origin(),R.unitDirection(),2.99)));
        assertEquals(Double.POSITIVE_INFINITY,face.distance(new Ray(new Vec(2,0,0),R.unitDirection(),16)));
        assertEquals(Double.POSITIVE_INFINITY,face.distance(new Ray(R.origin(),new Vec(0,0,-1),16)));
    }

    @Test void retainOnlyLocalUnobstructedGeometry() {
        for(boolean local:new boolean[]{false,true}){
            var stream=new ClickStream(R,local?3:6,local);
            var pass=stream.open(Assembler.Mode.TRIANGLES);
            pass.accept(-1,-1,3);pass.accept(1,-1,3);pass.accept(0,1,3);
            assertNull(stream.localFace(0,0,0));
        }
    }

    @Test void matchesPackedReference() {
        var rnd=new Random(517);
        for(int i=0;i<3000;i++) {
            double wall=rnd.nextDouble()*25;
            var stream=new ClickStream(R,wall,true);
            var batch=new Assembler.Batch(null);
            var mode=i%2==0?Assembler.Mode.QUADS:Assembler.Mode.TRIANGLES;
            var a=stream.open(mode);var b=stream.open(Assembler.Mode.QUADS);
            var c=batch.open(mode);var d=batch.open(Assembler.Mode.QUADS);
            for(int j=0;j<48;j++) {
                double x=rnd.nextInt(7)-3,y=rnd.nextInt(7)-3,z=rnd.nextInt(23);
                b.accept(x,y,z);d.accept(x,y,z);
                a.accept(-x,y,z);c.accept(-x,y,z);
            }
            var packed=batch.finish();
            assertEquals(Direct.first(R,packed,wall).orElse(null),stream.hit());
            LocalFace face=stream.localFace(0,0,0);
            if(stream.hit()==null)assertNull(face);
            else assertEquals(stream.hit().distance(),face.distance(R));
            assertEquals(packed.faceCount(),stream.faces());
        }
    }
}
