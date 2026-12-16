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

    @Test void matchesPackedReference() {
        var rnd=new Random(517);
        for(int i=0;i<3000;i++) {
            double wall=rnd.nextDouble()*25;
            var stream=new ClickStream(R,wall);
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
            assertEquals(packed.faceCount(),stream.faces());
        }
    }
}
